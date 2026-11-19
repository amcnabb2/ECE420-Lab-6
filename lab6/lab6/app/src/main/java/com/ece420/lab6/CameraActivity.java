package com.ece420.lab6;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.hardware.Camera;
import android.hardware.Camera.PreviewCallback;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
//import android.support.v7.app.AppCompatActivity;
// import android.util.Log;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.IOException;
import java.lang.Math;
// import java.util.List;

public class CameraActivity extends Activity implements SurfaceHolder.Callback {

    // UI Variable
    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private SurfaceView surfaceView2;
    private SurfaceHolder surfaceHolder2;
    private TextView textHelper;
    // Camera Variable
    private Camera camera;

    private int DQUEUE_SIZE = 9;
    private int[][] dqueue = new int[DQUEUE_SIZE][2]; // dqueue to hold past centers

    private int direction = -1;  // variable to hold what direction is detected for te finger
    private int change_count = 0; // variable to count how many new direction requests have come

    boolean previewing = false;
    private int width = 640;
    private int height = 480;
    // Kernels
    private double[][] kernelS = new double[][] { { -1, -1, -1 }, { -1, 9, -1 }, { -1, -1, -1 } };
    private double[][] kernelX = new double[][] { { 1, 0, -1 }, { 1, 0, -1 }, { 1, 0, -1 } };
    private double[][] kernelY = new double[][] { { 1, 1, 1 }, { 0, 0, 0 }, { -1, -1, -1 } };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFormat(PixelFormat.UNKNOWN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_camera);
        super.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);

        // Modify UI Text
        textHelper = (TextView) findViewById(R.id.Helper);
        if (MainActivity.appFlag == 1)
            textHelper.setText("Histogram Equalized Image");
        else if (MainActivity.appFlag == 2)
            textHelper.setText("Sharpened Image");
        else if (MainActivity.appFlag == 3)
            textHelper.setText("Edge Detected Image");

        // Setup Surface View handler
        surfaceView = (SurfaceView) findViewById(R.id.ViewOrigin);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);
        surfaceHolder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        surfaceView2 = (SurfaceView) findViewById(R.id.ViewHisteq);
        surfaceHolder2 = surfaceView2.getHolder();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // Must have to override native method
        return;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (!previewing) {
            camera = Camera.open();
            if (camera != null) {
                try {
                    // Modify Camera Settings
                    Camera.Parameters parameters = camera.getParameters();
                    parameters.setPreviewSize(width, height);
                    // Following lines could log possible camera resolutions, including
                    // 2592x1944;1920x1080;1440x1080;1280x720;640x480;352x288;320x240;176x144;
                    // List<Camera.Size> sizes = parameters.getSupportedPictureSizes();
                    // for(int i=0; i<sizes.size(); i++) {
                    // int height = sizes.get(i).height;
                    // int width = sizes.get(i).width;
                    // Log.d("size: ", Integer.toString(width) + ";" + Integer.toString(height));
                    // }
                    camera.setParameters(parameters);
                    camera.setDisplayOrientation(90);
                    camera.setPreviewDisplay(surfaceHolder);
                    camera.setPreviewCallback(new PreviewCallback() {
                        public void onPreviewFrame(byte[] data, Camera camera) {
                            // Lock canvas
                            Canvas canvas = surfaceHolder2.lockCanvas(null);
                            // Where Callback Happens, camera preview frame ready
                            onCameraFrame(canvas, data);
                            // Unlock canvas
                            surfaceHolder2.unlockCanvasAndPost(canvas);
                        }
                    });
                    camera.startPreview();
                    previewing = true;
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        // Cleaning Up
        if (camera != null && previewing) {
            camera.stopPreview();
            camera.setPreviewCallback(null);
            camera.release();
            camera = null;
            previewing = false;
        }
    }

    // Camera Preview Frame Callback Function
    protected void onCameraFrame(Canvas canvas, byte[] data) {

        Matrix matrix = new Matrix();
        matrix.postRotate(90);
        int retData[] = new int[width * height];

        // Apply different processing methods
        if (MainActivity.appFlag == 1) {
//            byte[] histeqData = histEq(data, width, height);
//            retData = yuv2rgb(histeqData);
            int[] rgb_data = yuv2rgb(data);
            int[] maskData = binaryMask(rgb_data, width, height);
            int[] morphData = morph(maskData, width, height,  3);
            // Find the center of mass of the tracker
            int[] massCenter = center(morphData, width, height);

            // Display coordinates
            textHelper.post(() -> {
                textHelper.setText("Center: (" + massCenter[0] + ", " + massCenter[1] + ")");
            });

            retData = morphData;

        } else if (MainActivity.appFlag == 2) {

            int[] sharpData = conv2(data, width, height, kernelS);
            retData = merge(sharpData, sharpData);
        } else if (MainActivity.appFlag == 3) {
            int[] xData = conv2(data, width, height, kernelX);
            int[] yData = conv2(data, width, height, kernelY);
            retData = merge(xData, yData);
        }

        // Create ARGB Image, rotate and draw
        Bitmap bmp = Bitmap.createBitmap(retData, width, height, Bitmap.Config.ARGB_8888);
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), matrix, true);
        canvas.drawBitmap(bmp, new Rect(0, 0, height, width), new Rect(0, 0, canvas.getWidth(), canvas.getHeight()),
                null);
    }

    // Helper function to convert YUV to RGB
    public int[] yuv2rgb(byte[] data) {
        final int frameSize = width * height;
        int[] rgb = new int[frameSize];

        for (int j = 0, yp = 0; j < height; j++) {
            int uvp = frameSize + (j >> 1) * width, u = 0, v = 0;
            for (int i = 0; i < width; i++, yp++) {
                int y = (0xff & ((int) data[yp])) - 16;
                y = y < 0 ? 0 : y;

                if ((i & 1) == 0) {
                    v = (0xff & data[uvp++]) - 128;
                    u = (0xff & data[uvp++]) - 128;
                }

                int y1192 = 1192 * y;
                int r = (y1192 + 1634 * v);
                int g = (y1192 - 833 * v - 400 * u);
                int b = (y1192 + 2066 * u);

                r = r < 0 ? 0 : r;
                r = r > 262143 ? 262143 : r;
                g = g < 0 ? 0 : g;
                g = g > 262143 ? 262143 : g;
                b = b < 0 ? 0 : b;
                b = b > 262143 ? 262143 : b;

                rgb[yp] = 0xff000000 | ((r << 6) & 0xff0000) | ((g >> 2) & 0xff00) | ((b >> 10) & 0xff);
            }
        }
        return rgb;
    }

    // Helper function to merge the results and convert GrayScale to RGB
    public int[] merge(int[] xdata, int[] ydata) {
        int size = height * width;
        int[] mergeData = new int[size];
        for (int i = 0; i < size; i++) {
            int p = (int) Math.sqrt((xdata[i] * xdata[i] + ydata[i] * ydata[i]) / 2);
            mergeData[i] = 0xff000000 | p << 16 | p << 8 | p;
        }
        return mergeData;
    }

    // Function for Histogram Equalization
    public byte[] histEq(byte[] data, int width, int height) {
        byte[] histeqData = new byte[data.length];
        int size = height * width;

        // Perform Histogram Equalization
        // Note that you only need to manipulate data[0:size] that corresponds to
        // luminance
        // The rest data[size:data.length] is for colorness that we handle for you
        // *********************** START YOUR CODE HERE **************************** //
        // Initialize histogram and cdf (all brightness values will be in 0-255 since 8 bit values)
        int[] histogram = new int[256];
        int[] cdf = new int[256];

        // Calculate the histogram by counting the number of occurrences of each value of each pixel
        for (int i = 0; i < size; i++) {
            int val = Byte.toUnsignedInt(data[i]);  // Extract the value of the pixel
            histogram[val] += 1;  // use that value to index into the histogram and increment that index
        }

        // Calculate the cdf by taking the cumulative sum of the histogram at each index
        int sum = 0;
        for (int i = 0; i < 256; i++) {
            sum += histogram[i];
            cdf[i] = sum;
        }

        // Find the minimum value of the cdf (minimum will be the first cdf value > 0 since
        // cdf is built cumulatively adding)
        int cdf_min = 0;
        for (int i = 0; i < 256; i++) {
            if (histogram[i] > 0) {
                cdf_min = cdf[i];
                break;
            }
        }

        // Calculate the normalization using the given equation on lab
        for (int i = 0; i < 256; i++) {
            histogram[i] = Math.round((float) (cdf[i] - cdf_min) / (width * height - 1) * (256 - 1));
        }
        // Apply the histogram to get the Histeq image
        for (int i = 0; i < size; i++) {
            histeqData[i] = (byte) histogram[Byte.toUnsignedInt(data[i])];
        }

        // *********************** End YOUR CODE HERE **************************** //
        // We copy the colorness part for you, do not modify if you want rgb images
        for (int i = size; i < data.length; i++) {
            histeqData[i] = data[i];
        }
        return histeqData;
    }


    public int[] conv2(byte[] data, int width, int height, double kernel[][]) {
    // Single Channel 2D convolution

        // 0 is black and 255 is white.
        int size = height * width;
        int[] convData = new int[size];

        // Perform single channel 2D Convolution
        // Note that you only need to manipulate data[0:size] that corresponds to
        // luminance
        // The rest data[size:data.length] is ignored since we only want grayscale
        // output
        // *********************** START YOUR CODE HERE **************************** //

        // Detect the type of kernel to determine whether we need to clamp the output.
        // Determined by the idea that weights of Edge-Detection kernels sum to 0
        //  while Sharpening Filter kernel weights sum to 1.
        // If edge kernel detected, we don't want to clamp the negative outputs since it loses information
        double kernel_sum = 0;
        for (int i = 0; i < 3; i++){
            for (int j = 0; j < 3; j++){
                kernel_sum += kernel[i][j];
            }
        }
        int minclamp = 0;
        if(kernel_sum == 0) {
            minclamp = -255;
        }

        // Perform convolution (the order of multiplying effectively flips the kernel in both axes)
        for (int i = 1; i < height - 1; i++) {
            for (int j = 1; j < width - 1; j++) {
                double top_left = Byte.toUnsignedInt(data[(i - 1) * width + j - 1]) * kernel[2][2];
                double top_middle = Byte.toUnsignedInt(data[(i - 1) * width + j]) * kernel[2][1];
                double top_right = Byte.toUnsignedInt(data[(i - 1) * width + j + 1]) * kernel[2][0];
                double middle_left = Byte.toUnsignedInt(data[i * width + j - 1]) * kernel[1][2];
                double middle_middle = Byte.toUnsignedInt(data[i * width + j]) * kernel[1][1];
                double middle_right = Byte.toUnsignedInt(data[i * width + j + 1]) * kernel[1][0];
                double bottom_left = Byte.toUnsignedInt(data[(i + 1) * width + j - 1]) * kernel[0][2];
                double bottom_middle = Byte.toUnsignedInt(data[(i + 1) * width + j]) * kernel[0][1];
                double bottom_right = Byte.toUnsignedInt(data[(i + 1) * width + j + 1]) * kernel[0][0];

                // Sum up all the individual kernel multiplications to get the single pixel value
                double sum = top_left + top_middle + top_right +
                        middle_left + middle_middle + middle_right +
                        bottom_left + bottom_middle + bottom_right;

                // Need to cast to integer since the calculations are doubles
                // Some information is lost but the value is close enough to be perceived
                int out = (int) sum;

                // Clamp data to 8 bit limits if no negatives in kernel to prep for merge
                // If there are negatives, we don't want to clamp the negatives since that loses information
                if (out < minclamp) {
                    out = minclamp;
                }

                // Clamp the values over 255 to avoid overflow no matter what
                if (out > 255) {
                    out = 255;
                }

                // Insert the pixel into the convolved image
                convData[i * width + j] = out;
            }
        }

        // *********************** End YOUR CODE HERE **************************** //
        return convData;
    }

    // Function for Binary masking for final project
    public int[] binaryMask(int[] data, int width, int height) {
        int num_pixels = width*height;
        int[] mask = new int[data.length];

        // Iterate through each pixel to make the mask
        for (int i = 0; i < height; i++){
            for (int j = 0; j < width; j++){
                int index = i * width + j;

                // Extract RGB values
                int R = (data[index] >> 16) & 0xFF;
                int G = (data[index] >> 8) & 0xFF;
                int B = data[index] & 0xFF;

                // Detect blue
                if (B > 80 && B > R * 1.5 && B > G * 1.2) {
                    mask[index] = data[index] | 0x00FFFFFF;
                } else {
                    mask[index] = data[index] & 0xFF000000;
                }
            }
        }
        return mask;
    }


    public int[] morph(int[] data, int width, int height, int scale){
        int num_pixels = width * height;
        int[] morphed_frame1 = new int[data.length];
        int[] morphed_frame2 = new int[data.length];


        // Erosion
        for (int i = 0; i < height; i++){
            for (int j = 0; j < width; j++){
                int index = i*width+j;
                int pixel = data[index];

                //if not part of the mask, expand to neighboring pixels
                if ((pixel & 0x00FFFFFF) != 0x00FFFFFF) {
                    for (int x = 0; x < 2*scale; x++){
                        for (int y = 0; y < 2*scale; y++){
                            int iter_x = j - scale + x;
                            int iter_y = i - scale + y;
                            if (iter_x >= 0 && iter_y >= 0 && iter_x < width && iter_y < height){
                                morphed_frame1[iter_y*width+iter_x] = data[iter_y*width+iter_x] & 0xFF000000;
                            }
                        }
                    }
                }
                else{
                    morphed_frame1[index] = pixel;
                }
            }
        }

        // Dilation (of 2x scale to account for closing dilation->erosion)
        for (int i = 0; i < height; i++){
            for (int j = 0; j < width; j++){
                int index = i*width+j;
                int pixel = morphed_frame1[index];

                //if part of the mask, expand to neighboring pixels
                if (pixel == 0xFFFFFFFF) {
                    for (int x = 0; x < 4*scale; x++){
                        for (int y = 0; y < 4*scale; y++){
                            int iter_x = j - 2*scale + x;
                            int iter_y = i - 2*scale + y;
                            if (iter_x >= 0 && iter_y >= 0 && iter_x < width && iter_y < height){
                                morphed_frame2[iter_y*width+iter_x] = morphed_frame1[iter_y*width+iter_x] | 0x00FFFFFF;
                            }
                        }
                    }
                }
                else{
                    morphed_frame2[index] = pixel;
                }
            }
        }

        // Erosion
        for (int i = 0; i < height; i++){
            for (int j = 0; j < width; j++){
                int index = i*width+j;
                int pixel = morphed_frame2[index];

                //if not part of the mask, expand to neighboring pixels
                if (pixel != 0xFFFFFFFF) {
                    for (int x = 0; x < scale; x++){
                        for (int y = 0; y < 2*scale; y++){
                            int iter_x = j - scale + x;
                            int iter_y = i - scale + y;
                            if (iter_x >= 0 && iter_y >= 0 && iter_x < width && iter_y < height){
                                morphed_frame1[iter_y*width+iter_x] = morphed_frame2[iter_y*width+iter_x] & 0xFF000000;
                            }
                        }
                    }
                }
                else{
                    morphed_frame1[index] = pixel;
                }
            }
        }

        return morphed_frame1;
    }

    // Function for returning the center of the detected mass
    public int[] center(int[] data, int width, int height){
        double sum_x = 0;
        double sum_y = 0;
        double mask_size = 0;

        // Find everywhere the mask is not black
        for (int i = 0; i < height; i++){
            for (int j = 0; j < width; j++){
                int pixel = data[i*width+j] & 0xFF;
                if (pixel > (byte)100){
                    sum_x += j;
                    sum_y += i;
                    mask_size += 1;
                }
            }
        }

        // Average the centers (indexes are weird to adjust for rotation of image)
        int[] center = new int[2];
        if (mask_size > 0){
            center[1] = (int)(sum_x / mask_size);
            center[0] = height -1 - (int)(sum_y / mask_size);
        }
        else{
            center[1] = -1;
            center[0] = -1;
        }
        return center;
    }

    // Function to initialize the size 9 double ended queue
    public void dqueue_insert(int[] center){
        // Shift everything in the queue over
        for(int i = DQUEUE_SIZE-2; i >= 0; i++){
            dqueue[i+1] = dqueue[i];
        }

        // Insert the new center at the head of the queue
        dqueue[0] = center;
    }

    /* Function to detect the rotation of the finger
    *  -1 = dqueue not full, need more time
    *  0  = finger stationary
    *  1  = clockwise
    *  2  = counterclockwise
    * */
    public int detect_rotation(){

        // Check if the dqueue has all valid data
        for (int i = 0; i < DQUEUE_SIZE; i++){
            if (dqueue[i][0] == -1){
                return -1;
            }
        }

        // Average in groups of 3 to find oldest position, middle oldest position, and newest position
        double x_new = (double)(dqueue[0][0]+dqueue[1][0]+dqueue[2][0])/3;
        double y_new = (double)(dqueue[0][1]+dqueue[1][1]+dqueue[2][1])/3;
        double x_middle = (double)(dqueue[3][0]+dqueue[4][0]+dqueue[5][0])/3;
        double y_middle = (double)(dqueue[3][1]+dqueue[4][1]+dqueue[5][1])/3;
        double x_old = (double)(dqueue[6][0]+dqueue[7][0]+dqueue[8][0])/3;
        double y_old = (double)(dqueue[6][1]+dqueue[7][1]+dqueue[8][1])/3;

        // Calculate the magnitude difference between the oldest and newest average to determine if stationary
        double separation = Math.sqrt((x_new-x_old)*(x_new-x_old) + (y_new-y_old)*(y_new-y_old));
        if (separation < 80)
            return 0;

        // Calculate the slopes from the oldest point average to middle point average and oldest point average to newest point average
        double old_to_mid_slope = 0;
        double old_to_new_slope = 0;

        if (x_new - x_middle != 0)   // Checking for slope of infinite
            old_to_mid_slope = (y_new-y_middle) / (x_new - x_middle);
        else
            old_to_mid_slope = Double.MAX_VALUE;

        if (x_new - x_old != 0)      // Checking for slope of infinite
            old_to_new_slope = (y_new - y_old) / (x_new - x_old);
        else
            old_to_new_slope = Double.MAX_VALUE;


        // Determine the rotation of the finger based off of slope
        if (old_to_mid_slope - old_to_new_slope > 0.2){
//            if (direction == 1 && change_count < 5)
        }
        else if (old_to_mid_slope - old_to_new_slope < -0.2){

        }


    return 0;
    }
}
